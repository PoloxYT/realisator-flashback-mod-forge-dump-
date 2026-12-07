package dev.replayforge.format;

import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Comparator;

/** Replay entièrement chargé en mémoire : horodatages (ms) + paquets bruts (id VarInt + données) + marqueurs. */
public final class ReplaySession {
    public final ReplayMetadata meta;
    public final List<Marker> markers;
    public final List<InventorySnapshot> inventory;
    private final Map<String, List<InventorySnapshot>> inventoryByPlayer = new HashMap<>();
    private final long[] times;
    private final byte[][] data;

    public ReplaySession(ReplayMetadata meta, long[] times, byte[][] data, List<Marker> markers,
                         List<InventorySnapshot> inventory) {
        this.meta = meta;
        this.times = times;
        this.data = data;
        this.markers = markers;
        this.inventory = inventory == null ? List.of() : List.copyOf(inventory);
        for (InventorySnapshot snapshot : this.inventory) {
            if (snapshot == null || snapshot.uuid == null) continue;
            inventoryByPlayer.computeIfAbsent(snapshot.uuid, k -> new ArrayList<>()).add(snapshot);
        }
        inventoryByPlayer.values().forEach(list -> list.sort(Comparator.comparingLong(s -> s.time)));
    }

    public InventorySnapshot inventoryAt(UUID uuid, long time) {
        if (uuid == null) return null;
        List<InventorySnapshot> list = inventoryByPlayer.get(uuid.toString());
        if (list == null || list.isEmpty()) return null;
        int lo = 0, hi = list.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).time <= time) lo = mid + 1;
            else hi = mid;
        }
        return lo > 0 ? list.get(lo - 1) : null;
    }

    public int count() { return times.length; }
    public long time(int i) { return times[i]; }
    public byte[] data(int i) { return data[i]; }

    /** Libère la mémoire d'un paquet brut une fois décodé. */
    public void release(int i) { data[i] = null; }

    public long duration() {
        long last = times.length == 0 ? 0 : times[times.length - 1];
        return Math.max(meta.duration, last);
    }
}
