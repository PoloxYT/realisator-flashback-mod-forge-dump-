package dev.replayforge.playback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Decodes recorded spawn/relative movement/absolute teleport into a continuous
 * image-time track. Works separately from the actual packet playback so block
 * interactions, entity events and replay seeking keep their original times.
 */
public final class RecordedMotionBuilder {
    private static final class Cursor {
        double x, y, z;
        float yaw, pitch;
        final List<RecordedEntityMotion.Sample> samples = new ArrayList<>();
        Cursor(double x, double y, double z, float yaw, float pitch) {
            this.x=x; this.y=y; this.z=z; this.yaw=yaw; this.pitch=pitch;
        }
        void add(double timeMs) {
            samples.add(new RecordedEntityMotion.Sample(timeMs,x,y,z,yaw,pitch));
        }
    }

    private final Map<Integer, Cursor> live = new HashMap<>();
    private final Map<Integer, List<RecordedEntityMotion.Sample>> history = new HashMap<>();

    public void spawn(int id, long ms, double x, double y, double z, float yaw, float pitch) {
        remove(id);
        Cursor c = new Cursor(x,y,z,yaw,pitch);
        live.put(id,c);
        c.add(ms);
    }

    public void teleport(int id, long ms, double x, double y, double z, float yaw, float pitch) {
        Cursor c = live.get(id);
        if (c == null) return; // ignore motions before their spawn packet
        c.x=x; c.y=y; c.z=z; c.yaw=yaw; c.pitch=pitch;
        c.add(ms);
    }

    public void move(int id, long ms, boolean hasPosition, short dx, short dy, short dz,
                     boolean hasRotation, float yaw, float pitch) {
        Cursor c = live.get(id);
        if (c == null) return;
        if (hasPosition) {
            // 1.20.1: relative entity deltas use 12 fractional bits.
            c.x += dx / 4096.0;
            c.y += dy / 4096.0;
            c.z += dz / 4096.0;
        }
        if (hasRotation) { c.yaw=yaw; c.pitch=pitch; }
        if (hasPosition || hasRotation) c.add(ms);
    }

    public void remove(int id) {
        Cursor c = live.remove(id);
        if (c != null && c.samples.size() >= 2) {
            // Do not connect a despawn to a later spawn with the same id.
            // Keep the last lifetime in that case. RecordedEntityMotion's
            // contains() prevents positions outside the lifetime.
            history.put(id, new ArrayList<>(c.samples));
        }
    }

    public Map<Integer, RecordedEntityMotion.Track> build() {
        for (int id : List.copyOf(live.keySet())) remove(id);
        Map<Integer, RecordedEntityMotion.Track> result = new HashMap<>();
        for (var entry : history.entrySet()) {
            if (entry.getValue().size() >= 2)
                result.put(entry.getKey(), new RecordedEntityMotion.Track(entry.getValue()));
        }
        return result;
    }
}
