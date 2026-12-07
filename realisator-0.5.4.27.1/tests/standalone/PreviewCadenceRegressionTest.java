import dev.replayforge.export.VideoClock;

/** Offline regression for the replay clock used by the preview-style exporter.
 * A packet can only be applied at a full 50ms simulation boundary; subframes
 * must not trigger extra packet work or ticks. */
public final class PreviewCadenceRegressionTest {
    private static int assertions;
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        for (int fps : new int[]{24,30,60,120}) {
            for (long start : new long[]{0,17,123,2300,10017}) {
                VideoClock c = new VideoClock(start, fps);
                long lastTick = Math.floorDiv(start,50L);
                long packetsTime = lastTick * 50;
                for (int i = 0; i < fps * 6; i++) {
                    long tick = c.simulationTick(i);
                    check(tick >= lastTick, "tick moved backwards");
                    long boundary = tick * 50L;
                    check(boundary >= packetsTime, "packet time moved backwards");
                    check(boundary <= c.timeMs(i) + 0.000001, "future packets visible");
                    check((boundary - packetsTime) % 50L == 0, "fractional packet boundary");
                    float partial = c.partialTick(i);
                    check(partial >= 0 && partial < 1, "partial tick out of range");
                    double reconstructed = boundary + partial * 50.0;
                    check(Math.abs(reconstructed - c.timeMs(i)) < 0.001, "partial tick not matched to camera time");
                    lastTick = tick;
                    packetsTime = boundary;
                }
            }
        }
        System.out.println("PASS " + assertions + " preview-cadence assertions");
    }
}
