import dev.replayforge.export.OfflineFramePlan;
import dev.replayforge.export.VideoClock;

/** Deterministic Flashback-style offline export frame plans, without Forge dependencies. */
public final class OfflineFramePlanRegressionTest {
    private static long count;
    private static void check(boolean ok, String why) {
        count++;
        if (!ok) throw new AssertionError(why);
    }
    public static void main(String[] args) {
        for (int fps : new int[]{24, 30, 60, 120}) {
            for (int offset : new int[]{0, 13, 113, 619, 13570}) {
                VideoClock c = new VideoClock(offset, fps);
                OfflineFramePlan prev = null;
                long tickAdvances = 0;
                for (int frame = 0; frame < fps * 11; frame++) {
                    OfflineFramePlan plan = OfflineFramePlan.at(c, frame);
                    check(plan.index() == frame, "frame index");
                    check(plan.simulationTick() == c.simulationTick(frame), "tick mapping");
                    check(plan.partialTick() == c.partialTick(frame), "partial mapping");
                    check(Math.abs(plan.timeMs() - c.timeMs(frame)) <= 1e-8, "time mapping");
                    check(plan.timeUs() == Math.round(c.timeMs(frame) * 1000.0), "video us");
                    check(plan.partialTick() >= 0f && plan.partialTick() < 1f, "bad fraction");
                    if (prev != null) {
                        check(plan.timeMs() > prev.timeMs(), "timestamps must increase");
                        check(plan.simulationTick() >= prev.simulationTick(), "world tick must not reverse");
                        check(plan.simulationTick() - prev.simulationTick() <= 1, "skip world tick");
                        tickAdvances += plan.simulationTick() - prev.simulationTick();
                    }
                    // Retry a warmup frame: the same request MUST be deterministic.
                    OfflineFramePlan retry = OfflineFramePlan.at(c, frame);
                    check(plan.equals(retry), "warmup retry differed");
                    prev = plan;
                }
                check(tickAdvances >= 219 && tickAdvances <= 220, "bad total 20TPS tick count");
            }
        }
        System.out.println("PASS: " + count + " export frame/tick determinism assertions");
    }
}
