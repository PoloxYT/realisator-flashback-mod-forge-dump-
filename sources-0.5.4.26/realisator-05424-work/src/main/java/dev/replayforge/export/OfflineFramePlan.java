package dev.replayforge.export;

/**
 * Single authoritative time specification for one output frame. The replay
 * server packets, Minecraft ticks, camera and GPU readback must agree on this
 * time. No reference to System.nanoTime() or the window's refresh rate.
 *
 * Flashback uses an offline server/client tick scheduler. Realisator does not
 * have Flashback's ReplayServer, but retains the same frame-driven principle.
 */
public record OfflineFramePlan(long index, double timeMs, long simulationTick,
                               float partialTick, long timeUs) {
    public static OfflineFramePlan at(VideoClock clock, long index) {
        long tick = clock.simulationTick(index);
        float partial = clock.partialTick(index);
        if (!(partial >= 0f && partial < 1f)) throw new IllegalStateException("Invalid sub-tick");
        double time = clock.timeMs(index);
        return new OfflineFramePlan(index, time, tick, partial, Math.round(time * 1000.0));
    }
}
