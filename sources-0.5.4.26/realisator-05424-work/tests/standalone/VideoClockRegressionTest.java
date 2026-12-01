import dev.replayforge.export.VideoClock;

/** Run with: javac -d /tmp/video-clock-test src/main/java/dev/replayforge/export/VideoClock.java
 * tests/standalone/VideoClockRegressionTest.java && java -cp /tmp/video-clock-test VideoClockRegressionTest */
public final class VideoClockRegressionTest {
    private static int checks;
    private static void check(boolean condition, String msg) {
        checks++;
        if (!condition) throw new AssertionError(msg);
    }
    public static void main(String[] args) {
        for (int fps : new int[]{24, 30, 60, 120}) {
            VideoClock clock = new VideoClock(500, fps);
            check(VideoClock.frameCount(500, 2500, fps) == fps * 2L, "2s count at " + fps);
            check(Math.abs(clock.timeMs(fps) - 1500) < 1.0e-7, "1s elapsed at " + fps);
            check(Math.abs(clock.timeMs(fps * 2L) - 2500) < 1.0e-7, "2s elapsed at " + fps);
            int tickCount = 0;
            long tick = clock.simulationTick(0);
            double previous = clock.timeMs(0);
            for (int f = 1; f < fps * 2; f++) {
                double now = clock.timeMs(f);
                check(now > previous, "non-monotonic frame " + f);
                check(clock.packetTimeMs(f) <= now, "packet ahead of frame " + f);
                check(clock.partialTick(f) >= 0f && clock.partialTick(f) < 1f, "bad interpolation " + f);
                long next = clock.simulationTick(f);
                tickCount += (int) (next - tick);
                tick = next;
                previous = now;
            }
            check(tickCount == 39, "40 ticks per 2s [first excluded] at " + fps + ": " + tickCount);
        }
        // Frame boundaries are rational numbers: no floating-point off-by-one tick.
        for (int fps : new int[]{24, 30, 60, 120}) {
            VideoClock clock = new VideoClock(0, fps);
            for (int f = 0; f < fps * 10; f++) {
                long numerator = f * 1000L;
                check(clock.packetTimeMs(f) == numerator / fps, "exact packet ms " + fps + ":" + f);
                check(clock.simulationTick(f) == numerator / (50L * fps), "exact tick " + fps + ":" + f);
                check(Math.abs(clock.partialTick(f) - ((numerator % (50L * fps)) / (50.0 * fps))) < 1e-6,
                        "exact tick fraction " + fps + ":" + f);
            }
        }
        // A first frame at an odd millisecond must also work.
        VideoClock offset = new VideoClock(123, 60);
        check(Math.abs(offset.timeMs(3) - 173.0) < 1e-6, "offset frame timing");
        check(Math.abs(offset.partialTick(3) - .46f) < 1e-5f, "offset partial ticks");
        System.out.println("PASS: " + checks + " deterministic video-timebase assertions");
    }
}
