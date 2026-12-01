package dev.replayforge.export;

/**
 * Exact rational frame clock for offline exports. Minecraft's 20 TPS simulation
 * is stepped in integer 50ms units; the camera and shader interpolation use the
 * unrounded video timestamp. Neither clock depends on wall-clock rendering speed.
 */
public final class VideoClock {
    private final long startMs;
    private final int fps;

    public VideoClock(long startMs, int fps) {
        if (startMs < 0 || fps < 1 || fps > 240) throw new IllegalArgumentException("Bad video timebase");
        this.startMs = startMs;
        this.fps = fps;
    }

    /** No early rounding to whole milliseconds. */
    public double timeMs(long frame) {
        if (frame < 0) throw new IllegalArgumentException("Negative frame");
        return startMs + frame * 1000.0 / fps;
    }

    /** Exact floor of video time in milliseconds, independent of FP rounding. */
    public long packetTimeMs(long frame) { return numerator(frame) / fps; }

    /** Exact target world tick on the 20 TPS Minecraft timeline. */
    public long simulationTick(long frame) { return numerator(frame) / (50L * fps); }

    /** Exact fractional Minecraft tick for each video frame. */
    public float partialTick(long frame) {
        return (float) ((numerator(frame) % (50L * fps)) / (50.0 * fps));
    }

    private long numerator(long frame) {
        if (frame < 0) throw new IllegalArgumentException("Negative frame");
        return Math.addExact(Math.multiplyExact(startMs, fps), Math.multiplyExact(frame, 1000L));
    }

    public static long frameCount(long startMs, long endMs, int fps) {
        if (endMs <= startMs || fps < 1 || fps > 240) throw new IllegalArgumentException("Invalid video range");
        return Math.max(1L, (long) Math.ceil((endMs - startMs) * fps / 1000.0 - 1.0e-10));
    }
}
