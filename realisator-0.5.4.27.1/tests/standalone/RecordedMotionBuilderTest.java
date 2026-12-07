import dev.replayforge.playback.RecordedEntityMotion;
import dev.replayforge.playback.RecordedMotionBuilder;

public class RecordedMotionBuilderTest {
    static int checks;
    static void near(double v, double e, double tol, String label) {
        checks++;
        if (!Double.isFinite(v) || Math.abs(v - e) > tol)
            throw new AssertionError(label + " value " + v + " expected " + e);
    }
    static void yes(boolean b, String label) {
        checks++;
        if (!b) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        var builder = new RecordedMotionBuilder();
        builder.spawn(51, 0, 10, 20, 30, 0, 0);
        builder.move(51, 50, true, (short)4096, (short)0, (short)0,
                false, 0, 0);
        builder.move(51, 100, true, (short)4096, (short)0, (short)0,
                true, 90, 0);
        builder.spawn(52, 0, 2, 2, 2, 0, 0);
        builder.teleport(52, 50, 2, 2, 3, 90, 0);
        builder.move(999, 40, true, (short)4096, (short)0, (short)0,
                false, 0, 0);
        var all = builder.build();
        yes(all.size() == 2, "two tracked actors");
        var a = all.get(51);
        var b = all.get(52);
        near(a.sample(25).x(), 10.5, 0.001, "relative interpolation");
        near(a.sample(75).x(), 11.5, 0.001, "second relative interpolation");
        near(b.sample(25).z(), 2.5, 0.001, "teleport movement");
        near(a.sample(100).yaw(), 90, 0.0001, "rotation");
        near(a.walkPhase(50) - a.walkPhase(0), 4, 0.001, "continuous walk phase");
        yes(a.walkSpeed(25) > 0, "moving legs speed");
        yes(!a.contains(101), "no interpolation beyond recorded lifetime");
        var jump = new RecordedMotionBuilder();
        jump.spawn(5, 0, 0, 0, 0, 0, 0);
        jump.teleport(5, 50, 50, 0, 0, 0, 0);
        near(jump.build().get(5).walkPhase(25), 0, 0.001,
                "long teleport not turned into frantic running");
        System.out.println("RecordedMotionBuilder tests passed: " + checks);
    }
}
