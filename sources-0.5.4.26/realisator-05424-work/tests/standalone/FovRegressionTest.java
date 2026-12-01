package test;

import dev.replayforge.edit.CameraPath;
import dev.replayforge.edit.Fov;
import dev.replayforge.edit.Interp;
import dev.replayforge.edit.Keyframe;
import java.util.List;

public final class FovRegressionTest {
    private static int checks;

    private static void eq(float expected, float actual, String label) {
        checks++;
        if (Math.abs(expected - actual) > 0.0001f) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }

    private static void inRange(float actual, String label) {
        checks++;
        if (!Float.isFinite(actual) || actual < Fov.MIN_DEGREES || actual > Fov.MAX_DEGREES) {
            throw new AssertionError(label + ": invalid FOV " + actual);
        }
    }

    public static void main(String[] args) {
        eq(5.0f, Fov.clamp(0.0, 70.0), "zero FOV clamps to minimum");
        eq(5.0f, Fov.clamp(-1000.0, 70.0), "negative FOV clamps to minimum");
        eq(170.0f, Fov.clamp(9999.0, 70.0), "oversized FOV clamps to maximum");
        eq(70.0f, Fov.clamp(Double.NaN, 70.0), "NaN uses fallback");
        eq(70.0f, Fov.clamp(Double.POSITIVE_INFINITY, 70.0), "infinity uses fallback");
        eq(70.0f, Fov.clamp(Double.NEGATIVE_INFINITY, Double.NaN), "invalid value and fallback use default");

        Keyframe huge = new Keyframe(0, 0, 0, 0, 0, 0, 0, 9999, Interp.SMOOTH);
        eq(170.0f, huge.fov(), "keyframe constructor clamps FOV");
        Keyframe nan = new Keyframe(1000, 0, 0, 0, 0, 0, 0, Float.NaN, Interp.SMOOTH);
        eq(70.0f, nan.fov(), "keyframe constructor rejects NaN");

        List<Keyframe> keys = List.of(
                new Keyframe(0, 0, 0, 0, 0, 0, 0, 5, Interp.SMOOTH),
                new Keyframe(1000, 10, 0, 0, 0, 0, 0, 170, Interp.SMOOTH),
                new Keyframe(2000, 20, 0, 0, 0, 0, 0, 5, Interp.SMOOTH));
        for (int t = 0; t <= 2000; t += 5) {
            inRange(CameraPath.sample(keys, t).fov(), "smooth FOV at " + t);
        }

        System.out.println("OK: " + checks + " FOV regression checks passed");
    }
}
